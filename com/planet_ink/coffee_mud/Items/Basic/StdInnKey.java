package com.planet_ink.coffee_mud.Items.Basic;
import com.planet_ink.coffee_mud.core.interfaces.*;
import com.planet_ink.coffee_mud.core.*;
import com.planet_ink.coffee_mud.core.collections.*;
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
   Copyright 2004-2026 Bo Zimmerman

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
public class StdInnKey extends StdKey implements InnKey
{
	@Override
	public String ID()
	{
		return "StdInnKey";
	}

	public ShopKeeper myShopkeeper=null;

	protected static final String	ROOM_SEPARATOR	= "\n";

	@Override
	public String getKey()
	{
		String key=super.getKey();
		if(key==null)
			return "";
		if(key.startsWith("-"))
			key=key.substring(1);
		final int x=key.indexOf(ROOM_SEPARATOR);
		if(x>=0)
			key=key.substring(x+ROOM_SEPARATOR.length());
		return key;
	}

	@Override
	public void setKey(final String keyName)
	{
		final String roomID=getRoomID();
		if(roomID.length()>0)
			super.miscText=roomID+ROOM_SEPARATOR+((keyName==null)?"":keyName);
		else
			super.miscText=keyName;
	}

	@Override
	public String getRoomID()
	{
		String text=super.getKey();
		if(text==null)
			return "";
		if(text.startsWith("-"))
			text=text.substring(1);
		final int x=text.indexOf(ROOM_SEPARATOR);
		if(x>=0)
			return text.substring(0,x);
		return "";
	}

	@Override
	public void setRoomID(final String roomID)
	{
		final String key=getKey();
		if((roomID==null)||(roomID.length()==0))
			super.miscText=key;
		else
			super.miscText=roomID+ROOM_SEPARATOR+key;
	}

	@Override
	public ShopKeeper getInnkeeper()
	{
		return myShopkeeper;
	}

	protected boolean isMyShopkeeper(final Environmental E)
	{
		if(E==null)
			return false;
		if(E==myShopkeeper)
			return true;
		if(myShopkeeper instanceof Ability)
		{
			final String id=((Ability)myShopkeeper).ID();
			if(E instanceof MOB)
			{
				final Ability A=((MOB)E).fetchEffect(id);
				return (A!=null)&&(A.ID().equals(id));
			}
			if(E instanceof Ability)
				return ((Ability)E).ID().equals(id);
		}
		return false;
	}

	public StdInnKey()
	{
		super();
		setName("a metal key");
		setDisplayText("a small metal key sits here.");
		setDescription("It says it goes to room 1.");

		material=RawMaterial.RESOURCE_STEEL;
		baseGoldValue=10;
		recoverPhyStats();
	}

	@Override
	public boolean tick(final Tickable ticking, final int tickID)
	{
		if(tickID==Tickable.TICKID_ITEM_BOUNCEBACK)
		{
			final ShopKeeper SK=this.myShopkeeper;
			this.destroyed=false;
			this.setContainer(null);
			if((owner()!=null)&&(owner()==SK))
				return false;
			if(owner()!=null)
				removeFromOwnerContainer();
			if(SK!=null)
			{
				final CoffeeShop shop=(SK instanceof Librarian)?((Librarian)SK).getBaseLibrary():SK.getShop();
				shop.addStoreInventory(this); // makes a copy
				destroy();
			}
			return false;
		}
		return true;
	}

	@Override
	public void hangOnRack(final ShopKeeper SK)
	{
		if(myShopkeeper==null)
		{
			myShopkeeper=SK;
			if(getRoomID().length()==0)
			{
				int y=0;
				for(final Iterator<Environmental> i=SK.getShop().getStoreInventory();i.hasNext();)
				{
					final Environmental E=i.next();
					if(E instanceof InnKey)
						y++;
				}
				setName("key to room "+(y+1));
				setDescription("The key goes to room "+(y+1)+", but will expire soon, so you better use it quickly! Give the key to your innkeeper, "+SK.name()+", when you leave.");
				setMiscText("INN"+(y+1));
			}
		}
	}

	@Override
	public void executeMsg(final Environmental myHost, final CMMsg msg)
	{
		super.executeMsg(myHost,msg);
		if(((msg.targetMinor()==CMMsg.TYP_GIVE)
		||(msg.targetMinor()==CMMsg.TYP_SELL))
		&&(myShopkeeper!=null)
		&&(isMyShopkeeper(msg.target()))
		&&(msg.tool()==this))
		{
			CMLib.threads().deleteTick(this,Tickable.TICKID_ITEM_BOUNCEBACK);
			myShopkeeper.getShop().addStoreInventory(this); //makes a copy
			destroy();
		}
	}

	@Override
	public boolean okMessage(final Environmental myHost, final CMMsg msg)
	{
		if(!super.okMessage(myHost,msg))
			return false;

		if(((msg.targetMinor()==CMMsg.TYP_GIVE)
		||(msg.targetMinor()==CMMsg.TYP_SELL))
		&&(msg.target() instanceof ShopKeeper)
		&&(myShopkeeper!=null)
		&&(msg.target()!=myShopkeeper)
		&&(msg.tool()==this))
		{
			CMLib.commands().postSay((MOB)msg.target(),msg.source(),L("I'm not interested."),false,false);
			return false;
		}
		else
		if((msg.sourceMinor()==CMMsg.TYP_GET)
		&&(myShopkeeper!=null)
		&&(isMyShopkeeper(msg.tool()))
		&&(msg.target()==this))
			CMLib.threads().startTickDown(this,Tickable.TICKID_ITEM_BOUNCEBACK,CMProps.getIntVar(CMProps.Int.TICKSPERMUDDAY));
		else
		if((msg.sourceMinor()==CMMsg.TYP_ENTER)
		&&(msg.target() instanceof Room)
		&&(owner()==msg.source())
		&&(msg.source().location() != null)
		&&(((Room)msg.target()).getArea()!=msg.source().location().getArea())
		&&(super.miscText!=null))
		{
			Area shopArea=CMLib.map().areaLocation(myShopkeeper);
			if((shopArea==null)&&(getRoomID().length()>0))
			{
				final Room targetRoom=CMLib.map().getRoom(getRoomID());
				if(targetRoom!=null)
					shopArea=targetRoom.getArea();
			}
			if((shopArea==((Room)msg.target()).getArea())||(shopArea==null))
			{
				if(super.miscText.startsWith("-"))
					super.miscText=super.miscText.substring(1);
			}
			else
			if(!super.miscText.startsWith("-"))
				super.miscText="-"+super.miscText;
		}
		return true;
	}
}
