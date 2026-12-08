package com.planet_ink.coffee_mud.Abilities.Common;
import com.planet_ink.coffee_mud.core.interfaces.*;
import com.planet_ink.coffee_mud.core.*;
import com.planet_ink.coffee_mud.core.collections.*;
import com.planet_ink.coffee_mud.Abilities.Skills.StdSkill;
import com.planet_ink.coffee_mud.Abilities.interfaces.*;
import com.planet_ink.coffee_mud.Areas.interfaces.*;
import com.planet_ink.coffee_mud.Behaviors.interfaces.*;
import com.planet_ink.coffee_mud.CharClasses.interfaces.*;
import com.planet_ink.coffee_mud.Commands.interfaces.*;
import com.planet_ink.coffee_mud.Common.interfaces.*;
import com.planet_ink.coffee_mud.Exits.interfaces.*;
import com.planet_ink.coffee_mud.Items.interfaces.*;
import com.planet_ink.coffee_mud.Libraries.interfaces.*;
import com.planet_ink.coffee_mud.Locales.interfaces.*;
import com.planet_ink.coffee_mud.MOBS.interfaces.*;
import com.planet_ink.coffee_mud.Races.interfaces.*;

import java.util.*;

/*
   Copyright 2026-2026 Bo Zimmerman

   Licensed under the Apache License, Version 2.0 (the "License");
   you may not use this file except in compliance with the License.
   You may obtain a copy of the License at

       http://www.apache.org/licenses/LICENSE-2.0

   Unless required by applicable law or agreed to in writing, software
   distributed under the License is distributed on an "AS IS" BASIS,
   WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
   See the License for the specific language governing permissions and
   limitations under the License.
*/
public class Moneychanging extends StdSkill
{
	@Override
	public String ID()
	{
		return "Moneychanging";
	}

	private final static String localizedName = CMLib.lang().L("Money Changing");

	@Override
	public String name()
	{
		return localizedName;
	}

	private static final String[] triggerStrings = I(new String[] { "MONEYCHANGE", "MONEYCHANGING" });

	@Override
	public String[] triggerStrings()
	{
		return triggerStrings;
	}

	@Override
	protected int canAffectCode()
	{
		return CAN_MOBS;
	}

	@Override
	protected int canTargetCode()
	{
		return 0;
	}

	@Override
	public int abstractQuality()
	{
		return Ability.QUALITY_INDIFFERENT;
	}

	@Override
	public int classificationCode()
	{
		return Ability.ACODE_COMMON_SKILL | Ability.DOMAIN_ECONOMIC;
	}

	@Override
	public int usageType()
	{
		return USAGE_MOVEMENT;
	}

	@Override
	public long flags()
	{
		return super.flags() | Ability.FLAG_NOORDERING;
	}

	/** the name of the container the monger keeps their change in, or "" for their own inventory */
	protected volatile String containerName = "";
	/** the percentage fee the monger charges for changing money */
	protected volatile double feePct = 0.0;

	@Override
	public void setMiscText(final String newMiscText)
	{
		super.setMiscText(newMiscText);
		containerName = CMParms.getParmStr(newMiscText, "CONTAINER", "");
		feePct = CMParms.getParmDouble(newMiscText, "FEE", 0.0);
		if(feePct < 0.0)
			feePct = 0.0;
	}

	@Override
	public String text()
	{
		return "CONTAINER=\"" + containerName + "\" FEE=" + feePct;
	}

	@Override
	public String displayText()
	{
		if(feePct <= 0.0)
			return L("(Money Changing)");
		return L("(Money Changing, @x1 fee)", CMath.toWholePct(feePct / 100.0));
	}

	/**
	 * The highest fee percentage this monger is trusted to charge, which is one
	 * percent for every level they have gained since learning the skill, as
	 * expressed by their adjusted level in this ability.  The Numismatically
	 * expertise raises that adjusted level, and so raises the fee.
	 * @param mob the mob using the skill
	 * @return the maximum fee percentage
	 */
	protected double getMaxFeePct(final MOB mob)
	{
		int levels = adjustedLevel(mob, 0);
		if(levels <= 0)
			return 0.0;
		if(levels > 50)
			levels = 50;
		return levels;
	}

	/**
	 * The currency of the area the monger is currently standing in.
	 * @param mob the mob using the skill
	 * @return the name of the local currency
	 */
	protected String getLocalCurrency(final MOB mob)
	{
		final Room R = mob.location();
		if(R != null)
			return CMLib.beanCounter().getCurrency(R);
		return CMLib.beanCounter().getCurrency(mob);
	}

	/**
	 * The container the monger keeps their change in, if any.
	 * @param mob the mob using the skill
	 * @param name the name of the container to look for
	 * @return the container, or null for the monger's inventory
	 */
	protected Container getChangeContainer(final MOB mob, final String name)
	{
		if(name.length() == 0)
			return null;
		final Item I = mob.findItem(null, name);
		if(I instanceof Container)
			return (Container)I;
		return null;
	}

	/**
	 * The absolute amount of the given value that the monger keeps as their fee.
	 * @param value the absolute value being exchanged
	 * @param pct the fee percentage to charge
	 * @return the fee amount
	 */
	protected double getFeeAmount(final double value, final double pct)
	{
		if((value <= 0.0) || (pct <= 0.0))
			return 0.0;
		return value * pct / 100.0;
	}

	/**
	 * The most the monger could possibly have to pay out for coins of the given
	 * value, which is the trade-in value plus their whole fee, since a mangled
	 * exchange can cost them their cut.
	 * @param value the absolute value being exchanged
	 * @param pct the fee percentage being charged
	 * @return the largest possible payout
	 */
	protected double getWorstPayout(final double value, final double pct)
	{
		return value + getFeeAmount(value, pct);
	}

	/**
	 * The amount the customer gets back for their coins.
	 * @param value the absolute value of the coins given
	 * @param pct the fee percentage to charge
	 * @return the absolute value paid back to the customer
	 */
	protected double getPayout(final double value, final double pct)
	{
		return value - getFeeAmount(value, pct);
	}

	/**
	 * The total absolute value of local currency the monger has on hand to make
	 * change with, from either their change container or their own inventory.
	 * This only ever reads the coins, because it is called while previewing a
	 * message, where nothing may be changed.
	 * @param monger the mob using the skill
	 * @param container the change container, or null for their inventory
	 * @param currency the local currency
	 * @return the absolute value on hand
	 */
	protected double getPurseValue(final MOB monger, final Container container, final String currency)
	{
		if(currency == null)
			return 0.0;
		double value = 0.0;
		for(int i = 0; i < monger.numItems(); i++)
		{
			final Item I = monger.getItem(i);
			if((I instanceof Coins)
			&&(I.container() == container)
			&&(CMLib.beanCounter().isCurrencyMatch(((Coins)I).getCurrency(), currency)))
				value += ((Coins)I).getTotalValue();
		}
		return value;
	}

	/**
	 * The actual value of the coins which can be made for the given amount in
	 * the given currency, which is always less than or equal to that amount,
	 * since whole coins are all that can be paid out.
	 * @param currency the currency to pay in, or null for none
	 * @param value the absolute value wanted
	 * @return the absolute value of the coins which will actually be paid out
	 */
	protected double getMakeableValue(final String currency, final double value)
	{
		if((currency == null) || (value <= 0.0))
			return 0.0;
		double makeable = 0.0;
		for(final Coins C : CMLib.beanCounter().makeAllCurrency(currency, value))
			makeable += C.getTotalValue();
		return makeable;
	}

	/**
	 * Tells the customer, and the monger if they are someone else, why an
	 * exchange will not be made.
	 * @param monger the mob using the skill
	 * @param customer the mob handing over coins
	 * @param str the message to deliver
	 */
	protected void sayNo(final MOB monger, final MOB customer, final String str)
	{
		customer.tell(monger, customer, null, str);
		if(customer != monger)
			monger.tell(monger, monger, null, str);
	}

	/**
	 * Previews every message in the room, so the whole test for whether this
	 * monger is even the consumer of the message is one short-circuiting
	 * condition, and the answer for every message which is not ours is handed
	 * back up the chain, exactly as it came in.
	 */
	@Override
	public boolean okMessage(final Environmental myHost, final CMMsg msg)
	{
		if((msg.targetMinor() == CMMsg.TYP_GIVE)
		&&(msg.target() == affected)
		&&(msg.tool() instanceof Coins)
		&&(msg.source() != affected)
		&&(msg.source() != null))
		{
			final MOB monger = (MOB)affected;
			final MOB customer = msg.source();
			final Coins coins = (Coins)msg.tool();
			final String localCurrency = getLocalCurrency(monger);
			if((!coins.amDestroyed())
			&&(coins.getTotalValue() > 0.0)
			&&(localCurrency != null)
			&&(!CMLib.beanCounter().isCurrencyMatch(localCurrency, coins.getCurrency()))
			&&(!CMSecurity.isAllowed(customer, customer.location(), CMSecurity.SecFlag.CMDROOMS)))
			{
				final MoneyLibrary.MoneyDefinition def = CMLib.beanCounter().getCurrencySet(coins.getCurrency());
				if((def != null) && (!def.canTrade()))
				{
					sayNo(monger, customer, L("@x1 won't trade in @x2.", monger.name(), coins.name()));
					return false;
				}
				final Container container = getChangeContainer(monger, containerName);
				if((containerName.length() > 0) && (container == null))
				{
					sayNo(monger, customer, L("@x1 has lost their change purse.", monger.name()));
					return false;
				}
				if(getMakeableValue(localCurrency, getPayout(coins.getTotalValue(), feePct)) <= 0.0)
				{
					sayNo(monger, customer, L("@x1 can't make change for @x2.", monger.name(), coins.name()));
					return false;
				}
				if(getPurseValue(monger, container, localCurrency) < getWorstPayout(coins.getTotalValue(), feePct))
				{
					sayNo(monger, customer, L("@x1 doesn't have enough local money on hand to change @x2.", monger.name(), coins.name()));
					return false;
				}
			}
		}
		return super.okMessage(myHost, msg);
	}

	/**
	 * Executes every message in the room, so the test for whether this monger
	 * is the consumer of the message is again one short-circuiting condition,
	 * and every message which is not ours goes straight back up the chain.
	 * Anything which moves coins or sends a message is deferred to a trailer,
	 * since the give is still being walked around the room while this runs.
	 */
	@Override
	public void executeMsg(final Environmental myHost, final CMMsg msg)
	{
		if((msg.targetMinor() == CMMsg.TYP_GIVE)
		&&(msg.target() == affected)
		&&(msg.tool() instanceof Coins)
		&&(msg.source() != affected)
		&&(msg.source() != null))
		{
			final MOB monger = (MOB)affected;
			final MOB customer = msg.source();
			final Coins coins = (Coins)msg.tool();
			final String localCurrency = getLocalCurrency(monger);
			if((coins.getTotalValue() > 0.0)
			&&(localCurrency != null)
			&&(!CMLib.beanCounter().isCurrencyMatch(localCurrency, coins.getCurrency()))
			&&(!customer.isMine(coins))
			&&(!CMSecurity.isAllowed(customer, customer.location(), CMSecurity.SecFlag.CMDROOMS)))
			{
				final String currency = coins.getCurrency();
				final double value = coins.getTotalValue();
				final String name = coins.name();
				msg.addTrailerRunnable(new Runnable()
				{
					@Override
					public void run()
					{
						doTheExchange(monger, customer, currency, value, name);
					}
				});
			}
		}
		super.executeMsg(myHost, msg);
	}

	/**
	 * Completes an exchange which has been previewed and accepted, by eating the
	 * coins that were handed over and paying the customer back out of the
	 * monger's own supply of local money.  This is always called from a message
	 * trailer, never from inside the message it is trading on.
	 * @param monger the mob using the skill
	 * @param customer the mob handing over coins
	 * @param currency the currency of the coins handed over
	 * @param value the absolute value of the coins handed over
	 * @param name the name of the coins handed over
	 */
	protected void doTheExchange(final MOB monger, final MOB customer, final String currency, final double value, final String name)
	{
		final Container container = getChangeContainer(monger, containerName);
		final String localCurrency = getLocalCurrency(monger);
		final double fee = getFeeAmount(value, feePct);
		int outcome = 0;
		double payout = value - fee;
		if(!proficiencyCheck(monger, 0, false))
		{
			if(CMLib.dice().rollPercentage() <= 10)
			{
				// a mangled exchange can cost the monger their whole cut, and then some
				outcome = 2;
				payout = value + (fee * (CMLib.dice().roll(1, 100, 0) / 100.0));
			}
			else
			{
				// a merely botched exchange means a random 0-99% of the fee, but the trade still happens
				outcome = 1;
				payout = value - (fee * (CMLib.dice().roll(1, 100, -1) / 100.0));
			}
		}
		payout = getMakeableValue(localCurrency, payout);
		if((monger.amDestroyed())
		||(customer.amDestroyed())
		||(monger.location() == null)
		||(localCurrency == null)
		||((containerName.length() > 0) && (container == null))
		||(getPurseValue(monger, container, localCurrency) < payout))
		{
			CMLib.beanCounter().subtractMoney(monger, container, currency, value);
			CMLib.beanCounter().giveSomeoneMoney(monger, customer, currency, value);
			sayNo(monger, customer, L("@x1 doesn't have enough local money on hand to change @x2.", monger.name(), name));
			return;
		}
		final String payoutStr = CMLib.beanCounter().nameCurrencyShort(monger, payout);
		if(outcome == 2)
			monger.location().show(monger, customer, null, CMMsg.MSG_OK_VISUAL, L("<S-NAME> fumble(s) @x1 into @x2 for <T-NAMESELF>.", name, payoutStr));
		else
			monger.location().show(monger, customer, null, CMMsg.MSG_OK_VISUAL, L("<S-NAME> count(s) out @x1 for @x2.", payoutStr, name));
		CMLib.beanCounter().subtractMoney(monger, container, localCurrency, payout);
		CMLib.beanCounter().giveSomeoneMoney(monger, customer, localCurrency, payout);
		monger.recoverPhyStats();
		customer.recoverPhyStats();
		if(outcome == 2)
		{
			monger.tell(L("You mangle the exchange, giving away @x1 for @x2.", payoutStr, name));
			customer.tell(L("@x1 mangles your exchange, paying you @x2 for @x3.", monger.name(), payoutStr, name));
		}
		else
		if(outcome == 1)
		{
			monger.tell(L("You botch the exchange, taking a smaller fee and giving away @x1 for @x2.", payoutStr, name));
			customer.tell(L("@x1 botches your exchange, but pays you @x2 for @x3.", monger.name(), payoutStr, name));
		}
		else
		{
			monger.tell(L("You change @x1 into @x2.", name, payoutStr));
			customer.tell(L("@x1 changes your @x2 into @x3.", monger.name(), name, payoutStr));
		}
	}

	@Override
	public boolean invoke(final MOB mob, final List<String> commands, final Physical givenTarget, final boolean auto, final int asLevel)
	{
		final List<String> cmds = new XVector<String>(commands);
		final Ability oldA = mob.fetchEffect(ID());
		if((cmds.size() > 0) && (cmds.get(0).equalsIgnoreCase("stop")))
		{
			if(oldA != null)
			{
				oldA.unInvoke();
				mob.recoverPhyStats();
				mob.tell(L("You stop changing money."));
			}
			else
				mob.tell(L("You are not changing money."));
			return true;
		}

		double newFee = 0.0;
		String newContainer = "";
		if(oldA instanceof Moneychanging)
		{
			newFee = ((Moneychanging)oldA).feePct;
			newContainer = ((Moneychanging)oldA).containerName;
		}

		for(int i = 0; i < cmds.size(); i++)
		{
			String numStr = cmds.get(i);
			if(numStr.endsWith("%"))
				numStr = numStr.substring(0, numStr.length() - 1);
			if((CMath.isInteger(numStr)) || (CMath.isDouble(numStr)))
			{
				newFee = CMath.s_double(numStr);
				cmds.remove(i);
				break;
			}
		}
		if(cmds.size() > 0)
		{
			newContainer = CMParms.combine(cmds, 0);
			if((newContainer.equalsIgnoreCase("none"))
			||(newContainer.equalsIgnoreCase("carried"))
			||(newContainer.equalsIgnoreCase("inventory")))
				newContainer = "";
		}

		if(newContainer.length() > 0)
		{
			final Container C = getChangeContainer(mob, newContainer);
			if(C == null)
			{
				mob.tell(L("You don't have a container called '@x1'.", newContainer));
				return false;
			}
			newContainer = C.name();
		}

		if(newFee < 0.0)
			newFee = 0.0;
		final double maxFee = getMaxFeePct(mob);
		if(newFee > maxFee)
		{
			mob.tell(L("You are not skilled enough to charge more than a @x1 fee.", CMath.toWholePct(maxFee / 100.0)));
			newFee = maxFee;
		}

		if((commands.size() == 0) && (oldA instanceof Moneychanging))
		{
			final Moneychanging M = (Moneychanging)oldA;
			if(M.containerName.length() == 0)
				mob.tell(L("You are changing money for a @x1 fee, using your carried coins.", CMath.toWholePct(M.feePct / 100.0)));
			else
				mob.tell(L("You are changing money for a @x1 fee, using the coins in '@x2'.", CMath.toWholePct(M.feePct / 100.0), M.containerName));
			return true;
		}

		if(!super.invoke(mob, commands, givenTarget, auto, asLevel))
			return false;

		final String feeStr = CMath.toWholePct(newFee / 100.0);
		final String doneMsg;
		if(newContainer.length() == 0)
			doneMsg = L("<S-NAME> prepare(s) to change money for a @x1 fee, using <S-HIS-HER> carried coins.", feeStr);
		else
			doneMsg = L("<S-NAME> prepare(s) to change money for a @x1 fee, using the coins in '@x2'.", feeStr, newContainer);
		final CMMsg msg = CMClass.getMsg(mob, null, this, CMMsg.MSG_QUIETMOVEMENT, doneMsg);
		if(!mob.location().okMessage(mob, msg))
			return false;
		mob.location().send(mob, msg);

		final Moneychanging A = (Moneychanging)this.copyOf();
		A.containerName = newContainer;
		A.feePct = newFee;
		A.setMiscText(A.text());
		if(oldA != null)
			mob.delEffect(oldA);
		mob.addEffect(A);
		mob.recoverPhyStats();
		return true;
	}
}
